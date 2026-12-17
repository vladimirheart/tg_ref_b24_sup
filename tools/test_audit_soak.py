"""Protocol checks for the native-SDK fixture; no Docker, JVM or real messenger."""
import importlib.util,json,os,threading,unittest
from pathlib import Path
from unittest.mock import patch

spec=importlib.util.spec_from_file_location('soak',Path(__file__).with_name('audit-soak-390.py'))
soak=importlib.util.module_from_spec(spec);spec.loader.exec_module(soak)


class NativeProviderProtocolTest(unittest.TestCase):
 def setUp(self):
  with patch.object(soak.base.Provider,'__init__',return_value=None):self.provider=soak.SdkProvider(None)
  self.provider.register('123:fixture','telegram');self.provider.register('max-fixture','max')
 def telegram(self,method,payload=None):
  return self.provider.response_payload('/bot123:fixture/'+method,json.dumps(payload or {}).encode(),{},1)
 def maximum(self,path,payload=None):
  return self.provider.response_payload(path,json.dumps(payload or {}).encode(),{'Authorization':'max-fixture'},2)
 def test_sdk_lowercase_and_camelcase_getme_both_return_a_user(self):
  for method in ['getme','getMe']:
   response=self.telegram(method);self.assertIsInstance(response['result'],dict)
   self.assertTrue(response['result']['is_bot']);self.assertGreater(response['result']['id'],0)
 def test_telegram_update_is_replayed_until_acknowledged_by_offset(self):
  self.provider.incoming('123:fixture',100,'initial problem')
  first=self.telegram('getupdates')['result'];self.assertEqual(len(first),1)
  self.assertEqual(self.telegram('getUpdates')['result'],first)
  # Avoid the intentional empty long-poll delay while checking acknowledgement.
  with patch.object(threading.Condition,'wait',return_value=True):
   self.assertEqual(self.telegram('getupdates',{'offset':first[0]['update_id']+1})['result'],[])
 def test_max_marker_acknowledges_only_returned_updates(self):
  self.provider.incoming('max-fixture',101,'initial problem')
  first=self.maximum('/updates?marker=0');self.assertEqual(len(first['updates']),1)
  self.assertEqual(self.maximum('/updates?marker=0')['updates'],first['updates'])
  with patch.object(threading.Condition,'wait',return_value=True):
   self.assertEqual(self.maximum('/updates?marker='+first['marker'])['updates'],[])
 def test_telegram_zero_timeout_probe_does_not_long_poll(self):
  with patch.object(threading.Condition,'wait',side_effect=AssertionError('zero-timeout probe must answer immediately')):
   self.assertEqual(self.telegram('getUpdates',{'timeout':0})['result'],[])
 def test_question_response_targets_the_same_guest(self):
  self.telegram('sendmessage',{'chat_id':102,'text':'Fixture question'})
  update=self.telegram('getupdates')['result'][0]
  self.assertEqual(update['message']['from']['id'],102)
  self.assertEqual(update['message']['text'],'Soak questionnaire answer')
  reply=self.maximum('/messages?user_id=103',{'text':'Fixture question'})
  self.assertEqual(reply['message']['recipient']['user_id'],103)
  self.assertEqual(self.maximum('/updates')['updates'][0]['message']['sender']['user_id'],103)
 def test_telegram_question_with_media_guidance_is_still_answered(self):
  self.telegram('sendmessage',{'chat_id':106,'text':'Fixture question\nA file can also be attached.'})
  self.assertEqual(self.telegram('getupdates')['result'][0]['message']['text'],'Soak questionnaire answer')
 def test_business_menu_echo_preserves_the_visible_selection(self):
  self.telegram('sendmessage',{'chat_id':104,'text':'Choose a business','reply_markup':json.dumps({'keyboard':[[{'text':'1. Fixture business'}]]})})
  self.assertEqual(self.telegram('getupdates')['result'][0]['message']['text'],'1. Fixture business')
  label='Fixture [012345abcdef:7]'
  self.maximum('/messages?user_id=105',{'text':'Choose a business','attachments':[{'payload':{'buttons':[[{'type':'message','text':label}]]}}]})
  self.assertEqual(self.maximum('/updates')['updates'][0]['message']['body']['text'],label)
 def test_process_telemetry_reads_own_pid(self):
  first=soak.process_memory(os.getpid());second=soak.process_memory(os.getpid())
  self.assertGreater(first['rss_bytes'],0);self.assertGreaterEqual(second['cpu_seconds'],first['cpu_seconds'])


if __name__=='__main__':unittest.main()
